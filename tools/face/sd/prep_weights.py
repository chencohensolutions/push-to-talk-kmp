"""Step 1: the source weights every later step loads from SLIM (default ~/Developer/face-sd-test/slim), as the face tests made them:
 - UNet: DisneyPixarCartoon768 and Realistic Vision 5.1 (noVAE) averaged 50/50, LCM-LoRA SD1.5 fused at 1.0 -> unet_fp16/,
   then weight-only int8 per output channel (unet_int8.safetensors). The exports use the int8 weights dequantised to fp16.
 - VAE: DisneyPixarCartoon768's -> vae_fp16/
 - CLIP ViT-H image encoder (h94/IP-Adapter models/image_encoder) -> image_encoder_fp16/ + image_encoder_int8.safetensors
 - text encoder: the two checkpoints' text encoders averaged 50/50 (assets.py encodes the stored prompts with it)
 - prompt_embeds.pt: {"fixed": (cond, uncond)} for the generic "a person" prompt (onnx/assets.py adds man/woman/glasses)
Usage: python prep_weights.py   (needs diffusers, transformers, peft, safetensors; Apple MPS or CPU)"""
import os, torch
from safetensors.torch import save_file

SLIM = os.environ.get("SLIM", os.path.expanduser("~/Developer/face-sd-test/slim"))
DT = torch.float16
PROMPT = ("passport photo, head and shoulders portrait, front view, facing the camera, looking straight at the camera, head centered, "
          "neck and top of the shoulders visible, plain simple crew-neck t-shirt, {}, plain light grey studio background, "
          "even soft frontal light, subtle 3d render")
NEG = ("big eyes, exaggerated features, younger, smooth plastic skin, moustache, beard, mole, text, extra people, blurry, deformed"
       ", wrinkles, harsh skin")
NEGP = ("room, interior, furniture, objects, window, plants, hand, fingers, collar flap, shirt collar, scarf, long neck, "
        "turned head, side view, looking away, tilted head, cropped head, dark background, shadow on background, " + NEG)


def blend(dst, src, w):  # dst <- (1-w)*dst + w*src
    sd, ss = dst.state_dict(), src.state_dict()
    assert sd.keys() == ss.keys()
    dst.load_state_dict({k: ((1 - w) * sd[k].float() + w * ss[k].float()).to(sd[k].dtype) for k in sd})


def qint8(sd):
    """weight-only int8: every >=2-D weight -> int8 per output channel + fp16 scale (max|w|/127); rest kept fp16."""
    q = {}
    for k, v in sd.items():
        if v.ndim >= 2 and k.endswith("weight"):
            w = v.float(); s = w.abs().flatten(1).amax(1).clamp(min=1e-8) / 127
            q[k + ".q"] = torch.round(w / s.view(-1, *[1] * (w.ndim - 1))).clamp(-127, 127).to(torch.int8)
            q[k + ".s"] = s.to(DT)
        else:
            q[k] = v.to(DT) if v.is_floating_point() else v
    return {k: v.contiguous() for k, v in q.items()}


def main():
    from diffusers import StableDiffusionPipeline, UNet2DConditionModel
    from transformers import CLIPTextModel, CLIPVisionModelWithProjection
    os.makedirs(SLIM, exist_ok=True)
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    pipe = StableDiffusionPipeline.from_pretrained("Yntec/DisneyPixarCartoon768", torch_dtype=DT, safety_checker=None,
                                                   requires_safety_checker=False, variant="fp16")
    R = "SG161222/Realistic_Vision_V5.1_noVAE"
    blend(pipe.unet, UNet2DConditionModel.from_pretrained(R, subfolder="unet", torch_dtype=DT), 0.5)
    blend(pipe.text_encoder, CLIPTextModel.from_pretrained(R, subfolder="text_encoder", torch_dtype=DT), 0.5)
    pipe.load_lora_weights("latent-consistency/lcm-lora-sdv1-5", adapter_name="lcm")
    pipe.to(dev)
    pe, ne = pipe.encode_prompt(PROMPT.format("a person"), dev, 1, True, NEGP)
    torch.save({"fixed": (pe.cpu(), ne.cpu())}, f"{SLIM}/prompt_embeds.pt")
    pipe.fuse_lora(lora_scale=1.0); pipe.unload_lora_weights(); pipe.to("cpu")
    pipe.unet.save_pretrained(f"{SLIM}/unet_fp16")
    pipe.vae.save_pretrained(f"{SLIM}/vae_fp16")
    save_file(qint8(pipe.unet.state_dict()), f"{SLIM}/unet_int8.safetensors")
    enc = CLIPVisionModelWithProjection.from_pretrained("h94/IP-Adapter", subfolder="models/image_encoder", torch_dtype=DT)
    enc.save_pretrained(f"{SLIM}/image_encoder_fp16")
    save_file(qint8(enc.state_dict()), f"{SLIM}/image_encoder_int8.safetensors")
    print("prep done:", SLIM)


if __name__ == "__main__":
    main()
